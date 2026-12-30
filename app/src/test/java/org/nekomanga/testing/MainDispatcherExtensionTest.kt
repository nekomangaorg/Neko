package org.nekomanga.testing

import io.mockk.mockk
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.RegisterExtension

class MainDispatcherExtensionTest {

    @Nested
    @ExtendWith(MainDispatcherExtension::class)
    inner class ExtendWithIsolation {

        @Test
        fun `given first test runs work on Dispatchers Main when virtual time advances then it does not leak`() =
            runTest {
                // Given
                var executed = false
                val job =
                    launch(Dispatchers.Main) {
                        delay(5_000L)
                        executed = true
                    }

                // When
                advanceTimeBy(5_000L)
                testScheduler.runCurrent()

                // Then
                assertTrue(executed)
                assertEquals(5_000L, testScheduler.currentTime)
                job.cancel()
            }

        @Test
        fun `given second test after first test when Dispatchers Main is used then scheduler starts at zero`() =
            runTest {
                // Given
                var ran = false

                // When
                CoroutineScope(Dispatchers.Main).launch { ran = true }

                // Then: fresh StandardTestDispatcher queues without running eagerly and has no
                // leftover state
                assertFalse(ran)
                assertEquals(0L, testScheduler.currentTime)
            }
    }

    @Nested
    inner class RegisterExtensionUnconfined {

        @JvmField
        @RegisterExtension
        val mainDispatcherExtension = MainDispatcherExtension(UnconfinedTestDispatcher())

        @Test
        fun `given explicit UnconfinedTestDispatcher when registered then exposes testDispatcher and installs it as Main`() {
            // Given
            var executedEagerly = false

            // When
            CoroutineScope(Dispatchers.Main).launch { executedEagerly = true }

            // Then
            assertNotNull(mainDispatcherExtension.testDispatcher)
            assertTrue(executedEagerly)
        }
    }

    @Nested
    inner class DirectLifecycle {

        @Test
        fun `given default extension when beforeEach runs twice then creates fresh TestDispatcher each time`() {
            // Given
            val extension = MainDispatcherExtension()
            val context = mockk<ExtensionContext>(relaxed = true)

            // When
            extension.beforeEach(context)
            val firstDispatcher: TestDispatcher = extension.testDispatcher
            val firstScheduler: TestCoroutineScheduler = firstDispatcher.scheduler
            firstScheduler.advanceTimeBy(1_234L)
            extension.afterEach(context)

            extension.beforeEach(context)
            val secondDispatcher: TestDispatcher = extension.testDispatcher
            val secondScheduler: TestCoroutineScheduler = secondDispatcher.scheduler
            extension.afterEach(context)

            // Then
            assertNotSame(firstDispatcher, secondDispatcher)
            assertNotSame(firstScheduler, secondScheduler)
            assertEquals(0L, secondScheduler.currentTime)
        }

        @Test
        fun `given extension installed Main when afterEach runs then Dispatchers Main is reset`() {
            // Given
            val unconfined = UnconfinedTestDispatcher()
            val extension = MainDispatcherExtension(unconfined)
            val context = mockk<ExtensionContext>(relaxed = true)
            extension.beforeEach(context)

            var ranWhileInstalled = false
            CoroutineScope(Dispatchers.Main).launch { ranWhileInstalled = true }
            assertTrue(ranWhileInstalled)

            // When
            extension.afterEach(context)

            // Then: after resetMain, Dispatchers.Main is reset to the uninitialized main dispatcher
            assertThrows(IllegalStateException::class.java) {
                Dispatchers.Main.dispatch(EmptyCoroutineContext, Runnable {})
            }
        }
    }
}

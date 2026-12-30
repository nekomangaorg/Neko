package org.nekomanga.testing

import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.get

class InjektResetExtensionTest {

    private class SampleDependency(val label: String)

    @Nested
    @ExtendWith(InjektResetExtension::class)
    inner class ExtendWithIsolation {

        @BeforeEach
        fun setUp() {
            // Registering the same singleton type in @BeforeEach succeeds for every test because
            // InjektResetExtension resets Injekt before @BeforeEach and after @AfterEach.
            Injekt.addSingleton(SampleDependency("fresh"))
        }

        @Test
        fun `given first test when resolving singleton then returns fresh instance`() {
            // When
            val dependency = Injekt.get<SampleDependency>()

            // Then
            assertEquals("fresh", dependency.label)
        }

        @Test
        fun `given second test when registering and resolving same singleton type then succeeds without leaking`() {
            // When
            val dependency = Injekt.get<SampleDependency>()

            // Then
            assertEquals("fresh", dependency.label)
        }
    }

    @Nested
    inner class DirectLifecycle {

        @Test
        fun `given singleton registered during test when afterEach runs then singleton is cleared`() {
            // Given
            val extension = InjektResetExtension()
            val context = mockk<ExtensionContext>(relaxed = true)
            extension.beforeEach(context)
            val original = SampleDependency("first")
            Injekt.addSingleton(original)
            assertEquals("first", Injekt.get<SampleDependency>().label)

            // When
            extension.afterEach(context)

            // Then
            assertThrows(RuntimeException::class.java) { Injekt.get<SampleDependency>() }

            // And re-registering after reset yields a distinct instance
            extension.beforeEach(context)
            val replacement = SampleDependency("second")
            Injekt.addSingleton(replacement)
            val resolved = Injekt.get<SampleDependency>()
            assertNotSame(original, resolved)
            assertEquals("second", resolved.label)
            extension.afterEach(context)
        }
    }
}

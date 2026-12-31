package org.nekomanga.testing

import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.registry.default.DefaultRegistrar

/**
 * JUnit 5 extension that resets the global [Injekt] scope for each test.
 *
 * Creates a fresh [InjektScope] before and after each test to prevent shared state across tests.
 */
class InjektResetExtension : BeforeEachCallback, AfterEachCallback {

    override fun beforeEach(context: ExtensionContext) {
        Injekt = InjektScope(DefaultRegistrar())
    }

    override fun afterEach(context: ExtensionContext) {
        Injekt = InjektScope(DefaultRegistrar())
    }
}

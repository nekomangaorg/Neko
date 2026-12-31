package org.nekomanga.testing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext

/**
 * JUnit 5 extension that replaces the main coroutine dispatcher for each test.
 *
 * Sets [Dispatchers.Main] to [testDispatcher] before each test and resets it after each test.
 */
class MainDispatcherExtension
private constructor(
    private val dispatcherFactory: (() -> TestDispatcher)?,
    initialDispatcher: TestDispatcher,
) : BeforeEachCallback, AfterEachCallback {

    constructor() :
        this(
            dispatcherFactory = { StandardTestDispatcher() },
            initialDispatcher = StandardTestDispatcher(),
        )

    constructor(
        testDispatcher: TestDispatcher,
    ) : this(dispatcherFactory = null, initialDispatcher = testDispatcher)

    var testDispatcher: TestDispatcher = initialDispatcher
        private set

    override fun beforeEach(context: ExtensionContext) {
        dispatcherFactory?.let { testDispatcher = it() }
        Dispatchers.setMain(testDispatcher)
    }

    override fun afterEach(context: ExtensionContext) {
        Dispatchers.resetMain()
    }
}

package org.nekomanga.presentation.screens.reader

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import eu.kanade.tachiyomi.ui.reader.settings.PageLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.nekomanga.R
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReaderPageLayoutDialogTest {

    private val viewRoots = mutableListOf<ViewRootForTest>()

    @Before
    fun setUp() {
        ViewRootForTest.onViewCreatedCallback = { viewRoots += it }
    }

    @After
    fun tearDown() {
        ViewRootForTest.onViewCreatedCallback = null
        viewRoots.clear()
    }

    @Test
    fun `given each supported layout when rendered then title and 3 options show accurate selection`() {
        val supportedLayouts =
            listOf(
                PageLayout.SINGLE_PAGE,
                PageLayout.DOUBLE_PAGES,
                PageLayout.SPLIT_PAGES,
            )

        supportedLayouts.forEach { expectedSelected ->
            viewRoots.clear()
            // Given
            val activity =
                renderDialog(
                    selectedLayout = expectedSelected,
                    onSelectLayout = {},
                    onDismiss = {},
                )

            // Then
            val nodes = allSemanticsNodes()
            val title = activity.getString(R.string.page_layout)
            assertTrue(
                nodes.any { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == title } ==
                        true
                },
            )

            val radioNodes = nodes.filter {
                it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton
            }
            assertEquals(3, radioNodes.size)

            supportedLayouts.forEach { layout ->
                val label = activity.getString(layout.stringRes)
                val matchingNode = radioNodes.firstOrNull { it.collectText() == label }
                assertTrue("Missing radio option for $layout", matchingNode != null)
                assertEquals(
                    layout == expectedSelected,
                    matchingNode!!.config.getOrNull(SemanticsProperties.Selected),
                )
            }

            val automaticLabel = activity.getString(PageLayout.AUTOMATIC.stringRes)
            assertFalse(radioNodes.any { it.collectText() == automaticLabel })
        }
    }

    @Test
    fun `given dialog open when selecting each option then invokes onSelectLayout and onDismiss`() {
        val supportedLayouts =
            listOf(
                PageLayout.SINGLE_PAGE,
                PageLayout.DOUBLE_PAGES,
                PageLayout.SPLIT_PAGES,
            )

        supportedLayouts.forEach { targetLayout ->
            viewRoots.clear()
            // Given
            val selectedLayouts = mutableListOf<PageLayout>()
            var dismissCount = 0
            val activity =
                renderDialog(
                    selectedLayout = PageLayout.SINGLE_PAGE,
                    onSelectLayout = { selectedLayouts += it },
                    onDismiss = { dismissCount++ },
                )

            // When
            val optionNode = findRadioOptionNode(activity.getString(targetLayout.stringRes))
            val handled = optionNode.config[SemanticsActions.OnClick].action?.invoke()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            // Then
            assertEquals(true, handled)
            assertEquals(listOf(targetLayout), selectedLayouts)
            assertEquals(1, dismissCount)
        }
    }

    @Test
    fun `given dialog open when clicking cancel then invokes onDismiss without selecting layout`() {
        // Given
        val selectedLayouts = mutableListOf<PageLayout>()
        var dismissCount = 0
        val activity =
            renderDialog(
                selectedLayout = PageLayout.DOUBLE_PAGES,
                onSelectLayout = { selectedLayouts += it },
                onDismiss = { dismissCount++ },
            )

        // When
        val cancelLabel = activity.getString(R.string.cancel)
        val cancelNode =
            allSemanticsNodes().first { node ->
                node.config.contains(SemanticsActions.OnClick) && node.collectText() == cancelLabel
            }
        val handled = cancelNode.config[SemanticsActions.OnClick].action?.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        // Then
        assertEquals(true, handled)
        assertTrue(selectedLayouts.isEmpty())
        assertEquals(1, dismissCount)
    }

    private fun renderDialog(
        selectedLayout: PageLayout,
        onSelectLayout: (PageLayout) -> Unit,
        onDismiss: () -> Unit,
    ): ComponentActivity {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val composeView =
            ComposeView(activity).apply {
                setContent {
                    MaterialTheme {
                        ReaderPageLayoutDialog(
                            selectedLayout = selectedLayout,
                            onSelectLayout = onSelectLayout,
                            onDismiss = onDismiss,
                        )
                    }
                }
            }
        activity.setContentView(composeView)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        return activity
    }

    private fun allSemanticsNodes(): List<SemanticsNode> = viewRoots.flatMap {
        it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
    }

    private fun findRadioOptionNode(label: String): SemanticsNode =
        allSemanticsNodes().first { node ->
            node.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton &&
                node.collectText() == label
        }

    private fun SemanticsNode.collectText(): String = buildString {
        config.getOrNull(SemanticsProperties.Text)?.forEach { append(it.text) }
        children.forEach { child -> append(child.collectText()) }
    }
}

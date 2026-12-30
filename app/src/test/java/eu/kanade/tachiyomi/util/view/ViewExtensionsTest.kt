package eu.kanade.tachiyomi.util.view

import android.view.View
import androidx.core.view.ViewCompat
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ViewExtensionsTest {

    @BeforeEach
    fun setUp() {
        mockkStatic(ViewCompat::class)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given attached view when requestApplyInsetsWhenAttached is called then requests insets immediately`() {
        // Given
        val view = mockk<View>()
        every { view.isAttachedToWindow } returns true
        every { view.requestApplyInsets() } just runs

        // When
        view.requestApplyInsetsWhenAttached()

        // Then
        verify(exactly = 1) { view.requestApplyInsets() }
        verify(exactly = 0) { view.addOnAttachStateChangeListener(any()) }
    }

    @Test
    fun `given detached view when requestApplyInsetsWhenAttached is called then requests insets on attach`() {
        // Given
        val view = mockk<View>()
        val listenerSlot = slot<View.OnAttachStateChangeListener>()
        every { view.isAttachedToWindow } returns false
        every { view.addOnAttachStateChangeListener(capture(listenerSlot)) } just runs
        every { view.requestApplyInsets() } just runs

        // When
        view.requestApplyInsetsWhenAttached()

        // Then
        verify(exactly = 0) { view.requestApplyInsets() }
        verify(exactly = 1) { view.addOnAttachStateChangeListener(any()) }

        // When view attaches and detaches
        listenerSlot.captured.onViewAttachedToWindow(view)
        listenerSlot.captured.onViewDetachedFromWindow(view)

        // Then
        verify(exactly = 1) { view.requestApplyInsets() }
    }

    @Test
    fun `given view when doOnApplyWindowInsetsCompat is called then snapshots padding registers listener and requests insets`() {
        // Given
        val view = mockk<View>()
        every { view.paddingLeft } returns 4
        every { view.paddingTop } returns 8
        every { view.paddingRight } returns 12
        every { view.paddingBottom } returns 16
        every { view.paddingStart } returns 20
        every { view.paddingEnd } returns 24
        every { view.isAttachedToWindow } returns true
        every { view.requestApplyInsets() } just runs
        every { ViewCompat.setOnApplyWindowInsetsListener(view, any()) } just runs

        // When
        view.doOnApplyWindowInsetsCompat { _, _, _ -> }

        // Then
        verify(exactly = 1) { view.paddingLeft }
        verify(exactly = 1) { view.paddingTop }
        verify(exactly = 1) { view.paddingRight }
        verify(exactly = 1) { view.paddingBottom }
        verify(exactly = 1) { view.paddingStart }
        verify(exactly = 1) { view.paddingEnd }
        verify(exactly = 1) { ViewCompat.setOnApplyWindowInsetsListener(view, any()) }
        verify(exactly = 1) { view.requestApplyInsets() }
    }

    @Test
    fun `given ViewPaddingState values when constructed then preserves all directional paddings`() {
        // Given / When
        val state = ViewPaddingState(left = 1, top = 2, right = 3, bottom = 4, start = 5, end = 6)

        // Then
        assertEquals(1, state.left)
        assertEquals(2, state.top)
        assertEquals(3, state.right)
        assertEquals(4, state.bottom)
        assertEquals(5, state.start)
        assertEquals(6, state.end)
    }
}

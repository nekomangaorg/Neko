package tachiyomi.core.preference

import android.content.SharedPreferences
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.jupiter.api.Test

class AndroidPreferenceTest {

    @Test
    fun `given StringPrimitive when setAndCommit succeeds then writes string and calls commit synchronously`() {
        // Given
        val sharedPreferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { sharedPreferences.edit() } returns editor
        every { editor.putString("mangadex_code_verifier", "verifier_value") } returns editor
        every { editor.commit() } returns true

        val preference =
            AndroidPreference.StringPrimitive(
                preferences = sharedPreferences,
                keyFlow = emptyFlow(),
                key = "mangadex_code_verifier",
                defaultValue = "",
            )

        // When
        val committed = preference.setAndCommit("verifier_value")

        // Then
        committed shouldBe true
        verify(exactly = 1) { editor.putString("mangadex_code_verifier", "verifier_value") }
        verify(exactly = 1) { editor.commit() }
        verify(exactly = 0) { editor.apply() }
    }

    @Test
    fun `given StringPrimitive when editor commit fails then setAndCommit returns false`() {
        // Given
        val sharedPreferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { sharedPreferences.edit() } returns editor
        every { editor.putString("mangadex_code_verifier", "verifier_value") } returns editor
        every { editor.commit() } returns false

        val preference =
            AndroidPreference.StringPrimitive(
                preferences = sharedPreferences,
                keyFlow = emptyFlow(),
                key = "mangadex_code_verifier",
                defaultValue = "",
            )

        // When
        val committed = preference.setAndCommit("verifier_value")

        // Then
        committed shouldBe false
        verify(exactly = 1) { editor.commit() }
    }

    @Test
    fun `given StringPrimitive when set is called then applies asynchronously without commit`() {
        // Given
        val sharedPreferences = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { sharedPreferences.edit() } returns editor
        every { editor.putString("key", "val") } returns editor
        justRun { editor.apply() }

        val preference =
            AndroidPreference.StringPrimitive(
                preferences = sharedPreferences,
                keyFlow = emptyFlow(),
                key = "key",
                defaultValue = "",
            )

        // When
        preference.set("val")

        // Then
        verify(exactly = 1) { editor.putString("key", "val") }
        verify(exactly = 1) { editor.apply() }
        verify(exactly = 0) { editor.commit() }
    }

    @Test
    fun `given custom Preference using default setAndCommit when called then delegates to set and returns true`() {
        // Given
        val state = MutableStateFlow("")
        val customPreference =
            object : Preference<String> {
                override fun key(): String = "custom"

                override fun get(): String = state.value

                override fun set(value: String) {
                    state.value = value
                }

                override fun isSet(): Boolean = state.value.isNotEmpty()

                override fun delete() {
                    state.value = ""
                }

                override fun defaultValue(): String = ""

                override fun changes(): Flow<String> = state

                override fun stateIn(scope: CoroutineScope): StateFlow<String> = state
            }

        // When
        val committed = customPreference.setAndCommit("persisted")

        // Then
        committed shouldBe true
        customPreference.get() shouldBe "persisted"
    }
}

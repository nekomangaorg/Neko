package eu.kanade.tachiyomi.ui.security

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.biometric.BiometricManager
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.slot
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.nekomanga.core.security.SecurityPreferences
import org.nekomanga.core.security.SecurityPreferences.SecureScreenMode
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.registry.default.DefaultRegistrar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SecureActivityDelegateTest {

    private lateinit var securityPreferences: SecurityPreferences
    private lateinit var activity: Activity
    private lateinit var biometricManager: BiometricManager

    @Before
    fun setup() {
        Injekt = InjektScope(DefaultRegistrar())
        Injekt.addSingleton(SecurityPreferences(InMemoryPreferenceStore()))

        val delegateField =
            SecureActivityDelegate::class.java.getDeclaredField("securityPreferences\$delegate")
        delegateField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        securityPreferences =
            (delegateField.get(SecureActivityDelegate) as Lazy<SecurityPreferences>).value
        securityPreferences.useBiometrics().set(false)
        securityPreferences.incognitoMode().set(false)
        securityPreferences.secureScreen().set(SecureScreenMode.NEVER)
        securityPreferences.lockAfter().set(0)
        securityPreferences.lastUnlock().set(0L)

        SecureActivityDelegate.locked = true
        AuthenticatorUtil.isAuthenticating = false

        activity = spyk(Robolectric.buildActivity(Activity::class.java).create().get())
        every { activity.startActivity(any(), any()) } just runs

        biometricManager = mockk()
        mockkStatic(BiometricManager::class)
        every { BiometricManager.from(activity) } returns biometricManager
    }

    @After
    fun tearDown() {
        SecureActivityDelegate.locked = true
        AuthenticatorUtil.isAuthenticating = false
        unmockkAll()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given biometrics enabled and success and app locked when promptLockIfNeeded then starts BiometricActivity with non-null options bundle`() {
        // Given
        securityPreferences.useBiometrics().set(true)
        securityPreferences.lockAfter().set(0)
        SecureActivityDelegate.locked = true
        every { biometricManager.canAuthenticate(AUTHENTICATORS) } returns
            BiometricManager.BIOMETRIC_SUCCESS

        val intentSlot = slot<Intent>()
        val optionsSlot = slot<Bundle>()

        // When
        SecureActivityDelegate.promptLockIfNeeded(activity)

        // Then
        verify(exactly = 1) { activity.startActivity(capture(intentSlot), capture(optionsSlot)) }
        assertEquals(BiometricActivity::class.java.name, intentSlot.captured.component?.className)
        assertNotNull(optionsSlot.captured)
    }

    @Test
    fun `given biometrics enabled but canAuthenticate fails when promptLockIfNeeded then disables useBiometrics and does not start activity`() {
        // Given
        securityPreferences.useBiometrics().set(true)
        securityPreferences.lockAfter().set(0)
        SecureActivityDelegate.locked = true
        every { biometricManager.canAuthenticate(AUTHENTICATORS) } returns
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE

        // When
        SecureActivityDelegate.promptLockIfNeeded(activity)

        // Then
        assertFalse(securityPreferences.useBiometrics().get())
        verify(exactly = 0) { activity.startActivity(any(), any()) }
        verify(exactly = 0) { activity.startActivity(any()) }
    }

    @Test
    fun `given isAuthenticating is true when promptLockIfNeeded then returns early without starting activity or mutating useBiometrics`() {
        // Given
        AuthenticatorUtil.isAuthenticating = true
        securityPreferences.useBiometrics().set(true)
        every { biometricManager.canAuthenticate(AUTHENTICATORS) } returns
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE

        // When
        SecureActivityDelegate.promptLockIfNeeded(activity)

        // Then
        assertTrue(securityPreferences.useBiometrics().get())
        verify(exactly = 0) { BiometricManager.from(any()) }
        verify(exactly = 0) { activity.startActivity(any(), any()) }
    }

    @Test
    fun `given null activity when promptLockIfNeeded then returns early without mutating useBiometrics`() {
        // Given
        securityPreferences.useBiometrics().set(true)

        // When
        SecureActivityDelegate.promptLockIfNeeded(null)

        // Then
        assertTrue(securityPreferences.useBiometrics().get())
        verify(exactly = 0) { BiometricManager.from(any()) }
    }

    @Test
    fun `given lockAfter is zero or negative when checking lock then locks immediately`() {
        // Given
        securityPreferences.useBiometrics().set(true)
        securityPreferences.lastUnlock().set(System.currentTimeMillis())
        SecureActivityDelegate.locked = true
        every { biometricManager.canAuthenticate(AUTHENTICATORS) } returns
            BiometricManager.BIOMETRIC_SUCCESS

        // When
        securityPreferences.lockAfter().set(0)
        val lockedAtZero = SecureActivityDelegate.shouldBeLocked()

        securityPreferences.lockAfter().set(-1)
        val lockedAtNegative = SecureActivityDelegate.shouldBeLocked()
        SecureActivityDelegate.promptLockIfNeeded(activity)

        // Then
        assertTrue(lockedAtZero)
        assertTrue(lockedAtNegative)
        verify(exactly = 1) { activity.startActivity(any(), any()) }
    }

    @Test
    fun `given locked is false when checking lock then does not lock or start activity`() {
        // Given
        securityPreferences.useBiometrics().set(true)
        securityPreferences.lockAfter().set(0)
        SecureActivityDelegate.locked = false
        every { biometricManager.canAuthenticate(AUTHENTICATORS) } returns
            BiometricManager.BIOMETRIC_SUCCESS

        // When
        val shouldLock = SecureActivityDelegate.shouldBeLocked()
        SecureActivityDelegate.promptLockIfNeeded(activity)

        // Then
        assertFalse(shouldLock)
        verify(exactly = 0) { activity.startActivity(any(), any()) }
    }

    @Test
    fun `given lastUnlock within lockAfter grace window when checking lock then does not lock or start activity`() {
        // Given
        securityPreferences.useBiometrics().set(true)
        securityPreferences.lockAfter().set(5)
        securityPreferences.lastUnlock().set(System.currentTimeMillis() - 60_000L)
        SecureActivityDelegate.locked = true
        every { biometricManager.canAuthenticate(AUTHENTICATORS) } returns
            BiometricManager.BIOMETRIC_SUCCESS

        // When
        val shouldLock = SecureActivityDelegate.shouldBeLocked()
        SecureActivityDelegate.promptLockIfNeeded(activity)

        // Then
        assertFalse(shouldLock)
        verify(exactly = 0) { activity.startActivity(any(), any()) }
    }

    @Test
    fun `given lastUnlock past lockAfter grace window when checking lock then locks and starts BiometricActivity`() {
        // Given
        securityPreferences.useBiometrics().set(true)
        securityPreferences.lockAfter().set(5)
        securityPreferences.lastUnlock().set(System.currentTimeMillis() - 6 * 60_000L)
        SecureActivityDelegate.locked = true
        every { biometricManager.canAuthenticate(AUTHENTICATORS) } returns
            BiometricManager.BIOMETRIC_SUCCESS

        // When
        val shouldLock = SecureActivityDelegate.shouldBeLocked()
        SecureActivityDelegate.promptLockIfNeeded(activity)

        // Then
        assertTrue(shouldLock)
        verify(exactly = 1) { activity.startActivity(any(), any()) }
    }

    @Test
    fun `given secureScreen ALWAYS when setSecure then sets FLAG_SECURE`() {
        // Given
        securityPreferences.secureScreen().set(SecureScreenMode.ALWAYS)
        securityPreferences.incognitoMode().set(false)

        // When
        SecureActivityDelegate.setSecure(activity)

        // Then
        val flags = activity.window.attributes.flags
        assertTrue((flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
    }

    @Test
    fun `given secureScreen INCOGNITO and incognitoMode on when setSecure then sets FLAG_SECURE`() {
        // Given
        securityPreferences.secureScreen().set(SecureScreenMode.INCOGNITO)
        securityPreferences.incognitoMode().set(true)

        // When
        SecureActivityDelegate.setSecure(activity)

        // Then
        val flags = activity.window.attributes.flags
        assertTrue((flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
    }

    @Test
    fun `given secureScreen INCOGNITO and incognitoMode off when setSecure then clears FLAG_SECURE`() {
        // Given
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        securityPreferences.secureScreen().set(SecureScreenMode.INCOGNITO)
        securityPreferences.incognitoMode().set(false)

        // When
        SecureActivityDelegate.setSecure(activity)

        // Then
        val flags = activity.window.attributes.flags
        assertEquals(0, flags and WindowManager.LayoutParams.FLAG_SECURE)
    }

    @Test
    fun `given secureScreen NEVER when setSecure then clears FLAG_SECURE even with incognitoMode on`() {
        // Given
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        securityPreferences.secureScreen().set(SecureScreenMode.NEVER)
        securityPreferences.incognitoMode().set(true)

        // When
        SecureActivityDelegate.setSecure(activity)

        // Then
        val flags = activity.window.attributes.flags
        assertEquals(0, flags and WindowManager.LayoutParams.FLAG_SECURE)
    }

    @Test
    fun `given null activity when setSecure then returns safely without throwing`() {
        // Given
        securityPreferences.secureScreen().set(SecureScreenMode.ALWAYS)

        // When
        SecureActivityDelegate.setSecure(null)
    }

    private companion object {
        const val AUTHENTICATORS =
            BiometricManager.Authenticators.DEVICE_CREDENTIAL or
                BiometricManager.Authenticators.BIOMETRIC_WEAK
    }
}

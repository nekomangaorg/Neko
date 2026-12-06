package org.nekomanga.presentation.screens.settings

import android.Manifest
import android.os.Build
import androidx.compose.runtime.saveable.SaverScope
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class LocalNetworkAccessTest {

    private val android16 =
        LocalNetworkAccessState(sdkInt = Build.VERSION_CODES.BAKLAVA, granted = false)
    private val android17 =
        LocalNetworkAccessState(sdkInt = Build.VERSION_CODES.CINNAMON_BUN, granted = false)

    @Test
    fun `Android 16 shows no row and signs in without asking`() {
        assertEquals(LocalNetworkRow.Hidden, android16.row)
        assertFalse(android16.needsPermission)
    }

    @Test
    fun `Android 17 without access shows the row and asks before signing in`() {
        assertEquals(LocalNetworkRow.Ask, android17.row)
        assertTrue(android17.needsPermission)
    }

    @Test
    fun `Android 17 with access shows no row and signs in without asking`() {
        val granted = android17.copy(granted = true)
        assertEquals(LocalNetworkRow.Hidden, granted.row)
        assertFalse(granted.needsPermission)
    }

    @Test
    fun `a grant hides the row`() {
        val state = android17.afterRequest(granted = true, shouldShowRationale = false)
        assertEquals(LocalNetworkRow.Hidden, state.row)
        assertFalse(state.wontAskAgain)
    }

    @Test
    fun `a denial the system will ask about again keeps the row asking`() {
        val state = android17.afterRequest(granted = false, shouldShowRationale = true)
        assertEquals(LocalNetworkRow.Ask, state.row)
    }

    @Test
    fun `a denial the system won't ask about again points the row to app settings`() {
        val state = android17.afterRequest(granted = false, shouldShowRationale = false)
        assertEquals(LocalNetworkRow.OpenSettings, state.row)
    }

    @Test
    fun `sign in still asks after the system stopped asking`() {
        val state = android17.afterRequest(granted = false, shouldShowRationale = false)
        assertTrue(state.needsPermission)
    }

    @Test
    fun `resume keeps pointing to app settings while the system still won't ask`() {
        val state =
            android17
                .copy(wontAskAgain = true)
                .afterResume(granted = false, shouldShowRationale = false)
        assertEquals(LocalNetworkRow.OpenSettings, state.row)
    }

    @Test
    fun `resume clears the app settings state once access is granted`() {
        val state =
            android17
                .copy(wontAskAgain = true)
                .afterResume(granted = true, shouldShowRationale = false)
        assertEquals(LocalNetworkRow.Hidden, state.row)
        assertFalse(state.wontAskAgain)
    }

    @Test
    fun `resume asks again once the system will show its dialog again`() {
        val state =
            android17
                .copy(wontAskAgain = true)
                .afterResume(granted = false, shouldShowRationale = true)
        assertEquals(LocalNetworkRow.Ask, state.row)
    }

    @Test
    fun `resume before any request keeps the row asking`() {
        // shouldShowRequestPermissionRationale is false before the first request too
        val state = android17.afterResume(granted = false, shouldShowRationale = false)
        assertEquals(LocalNetworkRow.Ask, state.row)
    }

    @Test
    fun `resume after access was revoked shows the row again`() {
        val state =
            android17.copy(granted = true).afterResume(granted = false, shouldShowRationale = false)
        assertEquals(LocalNetworkRow.Ask, state.row)
    }

    @Test
    fun `the holder points to app settings when a denial won't be asked about again`() {
        val access =
            LocalNetworkAccess(android17, isGranted = { false }, shouldShowRationale = { false })
        access.onRequestResult(granted = false)
        assertEquals(LocalNetworkRow.OpenSettings, access.state.row)
    }

    @Test
    fun `the holder keeps asking when the system will ask about a denial again`() {
        val access =
            LocalNetworkAccess(android17, isGranted = { false }, shouldShowRationale = { true })
        access.onRequestResult(granted = false)
        assertEquals(LocalNetworkRow.Ask, access.state.row)
    }

    @Test
    fun `refresh hides the row once access was allowed in app settings`() {
        var granted = false
        val access =
            LocalNetworkAccess(
                android17.copy(wontAskAgain = true),
                isGranted = { granted },
                shouldShowRationale = { false },
            )
        granted = true
        access.refresh()
        assertEquals(LocalNetworkRow.Hidden, access.state.row)
    }

    @Test
    fun `a saved holder keeps the app settings state and reads the grant again`() {
        val wontAsk =
            LocalNetworkAccess(
                android17.copy(wontAskAgain = true),
                isGranted = { false },
                shouldShowRationale = { false },
            )
        val saver =
            LocalNetworkAccess.saver(
                Build.VERSION_CODES.CINNAMON_BUN,
                isGranted = { false },
                shouldShowRationale = { false },
            )
        val saved = with(saver) { SaverScope { true }.save(wontAsk) }!!
        assertEquals(android17.copy(wontAskAgain = true), saver.restore(saved)!!.state)

        val grantedSaver =
            LocalNetworkAccess.saver(
                Build.VERSION_CODES.CINNAMON_BUN,
                isGranted = { true },
                shouldShowRationale = { false },
            )
        assertEquals(
            android17.copy(granted = true, wontAskAgain = true),
            grantedSaver.restore(saved)!!.state,
        )
    }

    @Test
    fun `the manifest declares ACCESS_LOCAL_NETWORK`() {
        val manifest =
            DocumentBuilderFactory.newInstance()
                .apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(File("src/main/AndroidManifest.xml"))
        val usesPermission = manifest.getElementsByTagName("uses-permission")
        val permissions =
            (0 until usesPermission.length).map {
                (usesPermission.item(it) as Element).getAttributeNS(ANDROID_NS, "name")
            }

        assertTrue("$permissions", Manifest.permission.ACCESS_LOCAL_NETWORK in permissions)
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}

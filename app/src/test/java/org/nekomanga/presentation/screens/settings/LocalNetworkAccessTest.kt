package org.nekomanga.presentation.screens.settings

import android.Manifest
import android.content.Context
import android.os.Build
import eu.kanade.tachiyomi.data.database.models.MergeType
import io.mockk.mockk
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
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
            LocalNetworkAccess(
                android17,
                isGranted = { false },
                shouldShowRationale = { false },
                markRequested = {},
            )
        access.onRequestResult(granted = false)
        assertEquals(LocalNetworkRow.OpenSettings, access.state.row)
    }

    @Test
    fun `the holder keeps asking when the system will ask about a denial again`() {
        val access =
            LocalNetworkAccess(
                android17,
                isGranted = { false },
                shouldShowRationale = { true },
                markRequested = {},
            )
        access.onRequestResult(granted = false)
        assertEquals(LocalNetworkRow.Ask, access.state.row)
    }

    @Test
    fun `a grant through the holder clears the app settings state`() {
        val access =
            LocalNetworkAccess(
                android17.copy(wontAskAgain = true),
                isGranted = { true },
                shouldShowRationale = { false },
                markRequested = {},
            )
        access.onRequestResult(granted = true)
        assertEquals(LocalNetworkRow.Hidden, access.state.row)
        assertFalse(access.state.wontAskAgain)
    }

    @Test
    fun `refresh hides the row once access was allowed in app settings`() {
        var granted = false
        val access =
            LocalNetworkAccess(
                android17.copy(wontAskAgain = true),
                isGranted = { granted },
                shouldShowRationale = { false },
                markRequested = {},
            )
        granted = true
        access.refresh()
        assertEquals(LocalNetworkRow.Hidden, access.state.row)
    }

    @Test
    fun `a newly opened screen points to app settings once the system stopped asking`() {
        val access = create(granted = false, shouldShowRationale = false, requested = true)
        assertEquals(LocalNetworkRow.OpenSettings, access.state.row)
    }

    @Test
    fun `a newly opened screen asks before the first request`() {
        // shouldShowRequestPermissionRationale is false before the first request too
        val access = create(granted = false, shouldShowRationale = false, requested = false)
        assertEquals(LocalNetworkRow.Ask, access.state.row)
    }

    @Test
    fun `a newly opened screen asks while the system will show its dialog`() {
        val access = create(granted = false, shouldShowRationale = true, requested = true)
        assertEquals(LocalNetworkRow.Ask, access.state.row)
    }

    @Test
    fun `a newly opened screen with access shows no row`() {
        val access = create(granted = true, shouldShowRationale = false, requested = true)
        assertEquals(LocalNetworkRow.Hidden, access.state.row)
        assertFalse(access.state.wontAskAgain)
    }

    @Test
    fun `the next screen knows the system stopped asking`() {
        var requested = false
        val first =
            LocalNetworkAccess.create(
                sdkInt = Build.VERSION_CODES.CINNAMON_BUN,
                isGranted = { false },
                shouldShowRationale = { false },
                wasRequested = { requested },
                markRequested = { requested = true },
            )
        first.onRequestResult(granted = false)

        val next =
            LocalNetworkAccess.create(
                sdkInt = Build.VERSION_CODES.CINNAMON_BUN,
                isGranted = { false },
                shouldShowRationale = { false },
                wasRequested = { requested },
                markRequested = { requested = true },
            )
        assertEquals(LocalNetworkRow.OpenSettings, next.state.row)
    }

    @Test
    fun `Android 16 never checks the permission`() {
        var checks = 0
        val access =
            LocalNetworkAccess.create(
                sdkInt = Build.VERSION_CODES.BAKLAVA,
                isGranted = {
                    checks++
                    false
                },
                shouldShowRationale = {
                    checks++
                    false
                },
                wasRequested = {
                    checks++
                    true
                },
                markRequested = {},
            )
        access.refresh()
        assertEquals(LocalNetworkRow.Hidden, access.state.row)
        assertEquals(0, checks)
    }

    @Test
    fun `the manifest declares ACCESS_LOCAL_NETWORK`() {
        val manifest =
            DocumentBuilderFactory.newInstance()
                .apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(
                    File("src/main/AndroidManifest.xml").takeIf(File::exists)
                        ?: File("app/src/main/AndroidManifest.xml"),
                )
        val usesPermission = manifest.getElementsByTagName("uses-permission")
        val permissions =
            (0 until usesPermission.length).map {
                (usesPermission.item(it) as Element).getAttributeNS(ANDROID_NS, "name")
            }

        assertTrue(Manifest.permission.ACCESS_LOCAL_NETWORK in permissions, "$permissions")
    }

    @Test
    fun `needsLocalNetworkHint for Komga and Suwayomi on Android 17 without access`() {
        assertTrue(
            needsLocalNetworkHint(
                MergeType.Komga,
                Build.VERSION_CODES.CINNAMON_BUN,
                granted = false,
            ),
        )
        assertTrue(
            needsLocalNetworkHint(
                MergeType.Suwayomi,
                Build.VERSION_CODES.CINNAMON_BUN,
                granted = false,
            ),
        )
    }

    @Test
    fun `needsLocalNetworkHint is false once access is granted`() {
        assertFalse(
            needsLocalNetworkHint(
                MergeType.Komga,
                Build.VERSION_CODES.CINNAMON_BUN,
                granted = true,
            ),
        )
    }

    @Test
    fun `needsLocalNetworkHint is false below Android 17`() {
        assertFalse(
            needsLocalNetworkHint(MergeType.Komga, Build.VERSION_CODES.BAKLAVA, granted = false),
        )
    }

    @Test
    fun `needsLocalNetworkHint is false for MangaDex and other merge sources`() {
        assertFalse(needsLocalNetworkHint(null, Build.VERSION_CODES.CINNAMON_BUN, granted = false))
        assertFalse(
            needsLocalNetworkHint(
                MergeType.MangaBall,
                Build.VERSION_CODES.CINNAMON_BUN,
                granted = false,
            ),
        )
    }

    @Test
    fun `needsLocalNetworkHint checks no permission below Android 17`() {
        // Build.VERSION.SDK_INT is 0 in unit tests, and a strict mock fails on any call
        assertFalse(mockk<Context>().needsLocalNetworkHint(MergeType.Komga))
    }

    private fun create(granted: Boolean, shouldShowRationale: Boolean, requested: Boolean) =
        LocalNetworkAccess.create(
            sdkInt = Build.VERSION_CODES.CINNAMON_BUN,
            isGranted = { granted },
            shouldShowRationale = { shouldShowRationale },
            wasRequested = { requested },
            markRequested = {},
        )

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}

package com.devcop.app.masque

import com.devcop.app.data.VpnSettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitTunnelConfigTest {

    private val selfPkg = "com.devcop.app"

    @Test
    fun disabledOrEmptySelectionDisallowsOnlySelfPackage() {
        val disabled = SplitTunnelConfig.resolvePlan(
            enabled = false,
            mode = SplitTunnelConfig.MODE_BYPASS,
            selectedPackages = setOf("com.android.chrome"),
            selfPackageName = selfPkg
        )
        assertEquals(TunAppFilterPlan.DisallowApps(setOf(selfPkg)), disabled)

        val emptyOnly = SplitTunnelConfig.resolvePlan(
            enabled = true,
            mode = SplitTunnelConfig.MODE_ONLY,
            selectedPackages = emptySet(),
            selfPackageName = selfPkg
        )
        assertEquals(TunAppFilterPlan.DisallowApps(setOf(selfPkg)), emptyOnly)
    }

    @Test
    fun bypassModeDisallowsSelectedAppsPlusSelfPackage() {
        val plan = SplitTunnelConfig.resolvePlan(
            enabled = true,
            mode = SplitTunnelConfig.MODE_BYPASS,
            selectedPackages = setOf("com.android.chrome", " ", selfPkg, "org.telegram.messenger"),
            selfPackageName = selfPkg
        )
        assertEquals(
            TunAppFilterPlan.DisallowApps(setOf("com.android.chrome", "org.telegram.messenger", selfPkg)),
            plan
        )
    }

    @Test
    fun onlyModeAllowsOnlySelectedAppsAndExcludesSelfPackage() {
        val plan = SplitTunnelConfig.resolvePlan(
            enabled = true,
            mode = SplitTunnelConfig.MODE_ONLY,
            selectedPackages = setOf("com.android.chrome", selfPkg),
            selfPackageName = selfPkg
        )
        assertTrue(plan is TunAppFilterPlan.AllowApps)
        val allowed = (plan as TunAppFilterPlan.AllowApps).packages
        assertEquals(setOf("com.android.chrome"), allowed)
        assertFalse(selfPkg in allowed)
    }

    @Test
    fun settingsBackwardCompatibilityDefaultsSplitTunnelOff() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val legacyJson = """{"themeMode":"Dark","accentColor":"Indigo"}"""
        val decoded = json.decodeFromString<VpnSettings>(legacyJson)
        assertFalse(decoded.splitTunnelEnabled)
        assertEquals(SplitTunnelConfig.MODE_BYPASS, decoded.splitTunnelMode)
        assertTrue(decoded.splitTunnelApps.isEmpty())

        val roundTrip = json.decodeFromString<VpnSettings>(
            json.encodeToString(
                decoded.copy(
                    splitTunnelEnabled = true,
                    splitTunnelMode = SplitTunnelConfig.MODE_ONLY,
                    splitTunnelApps = setOf("com.android.chrome")
                )
            )
        )
        assertTrue(roundTrip.splitTunnelEnabled)
        assertEquals(SplitTunnelConfig.MODE_ONLY, roundTrip.splitTunnelMode)
        assertEquals(setOf("com.android.chrome"), roundTrip.splitTunnelApps)
    }
}

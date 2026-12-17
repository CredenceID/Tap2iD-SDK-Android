package com.credenceid.sample.common

import android.Manifest
import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runs as a plain JVM test: [RequiredPermissions] only reads compile-time String and Int
 * constants, so no Android runtime is involved and every platform level can be exercised
 * regardless of what the test happens to run on.
 */
class RequiredPermissionsTest {

    @Test
    fun cameraAndLocationAreRequiredOnEveryVersion() {
        listOf(API_29, API_31, API_33, API_35).forEach { sdk ->
            val permissions = RequiredPermissions.forSdk(sdk)

            assertTrue("CAMERA missing on API $sdk", Manifest.permission.CAMERA in permissions)
            assertTrue(
                "ACCESS_FINE_LOCATION missing on API $sdk",
                Manifest.permission.ACCESS_FINE_LOCATION in permissions,
            )
        }
    }

    /**
     * Regression guard: location was checked on every version but only requested below API 31,
     * so on newer versions the check could never pass.
     */
    @Test
    fun locationIsRequestedOnApi31AndAbove() {
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in RequiredPermissions.forSdk(API_31))
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in RequiredPermissions.forSdk(API_33))
    }

    @Test
    fun bluetoothRuntimePermissionsOnlyFromApi31() {
        val onApi29 = RequiredPermissions.forSdk(API_29)
        assertFalse(Manifest.permission.BLUETOOTH_SCAN in onApi29)
        assertFalse(Manifest.permission.BLUETOOTH_CONNECT in onApi29)
        assertFalse(Manifest.permission.BLUETOOTH_ADVERTISE in onApi29)

        val onApi31 = RequiredPermissions.forSdk(API_31)
        assertTrue(Manifest.permission.BLUETOOTH_SCAN in onApi31)
        assertTrue(Manifest.permission.BLUETOOTH_CONNECT in onApi31)
        assertTrue(Manifest.permission.BLUETOOTH_ADVERTISE in onApi31)
    }

    /**
     * NEARBY_WIFI_DEVICES arrived in API 33. It was once requested from API 31,
     * where the platform does not know it and the request yields a permanent denial.
     */
    @Test
    fun nearbyWifiDevicesOnlyFromApi33() {
        assertFalse(Manifest.permission.NEARBY_WIFI_DEVICES in RequiredPermissions.forSdk(API_31))
        assertFalse(Manifest.permission.NEARBY_WIFI_DEVICES in RequiredPermissions.forSdk(API_32))
        assertTrue(Manifest.permission.NEARBY_WIFI_DEVICES in RequiredPermissions.forSdk(API_33))
    }

    /** Install-time permissions must not be requested at runtime; it achieves nothing. */
    @Test
    fun legacyInstallTimeBluetoothPermissionsAreNotRequested() {
        listOf(API_29, API_31, API_33).forEach { sdk ->
            val permissions = RequiredPermissions.forSdk(sdk)
            assertFalse("BLUETOOTH requested on API $sdk", Manifest.permission.BLUETOOTH in permissions)
            assertFalse(
                "BLUETOOTH_ADMIN requested on API $sdk",
                Manifest.permission.BLUETOOTH_ADMIN in permissions,
            )
        }
    }

    @Test
    fun containsNoDuplicates() {
        listOf(API_29, API_31, API_33).forEach { sdk ->
            val permissions = RequiredPermissions.forSdk(sdk)
            assertEquals(
                "Duplicate permissions on API $sdk: $permissions",
                permissions.distinct().size,
                permissions.size,
            )
        }
    }

    @Test
    fun describeReturnsSomethingReadableForEveryRequiredPermission() {
        RequiredPermissions.forSdk(API_33).forEach { permission ->
            val description = RequiredPermissions.describe(permission)
            assertTrue(
                "No description for $permission",
                description.isNotBlank() && description != permission,
            )
        }
    }

    /** Unknown permissions still render as something, rather than blank. */
    @Test
    fun describeFallsBackToTheShortNameForUnknownPermissions() {
        assertEquals("SOME_NEW_PERMISSION", RequiredPermissions.describe("android.permission.SOME_NEW_PERMISSION"))
    }

    private companion object {
        const val API_29 = Build.VERSION_CODES.Q
        const val API_31 = Build.VERSION_CODES.S
        const val API_32 = Build.VERSION_CODES.S_V2
        const val API_33 = Build.VERSION_CODES.TIRAMISU
        const val API_35 = 35
    }
}

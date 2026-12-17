package com.credenceid.sample.common

import android.Manifest
import android.os.Build

/**
 * The runtime permissions this sample needs, resolved for the running platform version.
 *
 * The one list behind both the request and the "is it granted?" check, so the two cannot
 * disagree.
 *
 * Only runtime permissions belong here. `BLUETOOTH` and `BLUETOOTH_ADMIN` are install-time
 * permissions on API 30 and below, so requesting them at runtime achieves nothing.
 */
object RequiredPermissions {

    /**
     * @param sdkInt platform level to resolve against; injectable so the mapping can be
     *   tested for versions other than the one the test happens to run on.
     * @return the permissions to request at runtime on that level.
     */
    fun forSdk(sdkInt: Int = Build.VERSION.SDK_INT): List<String> = buildList {
        // QR code and PDF417 scanning.
        add(Manifest.permission.CAMERA)

        // Wi-Fi Aware needs location on every version, and BLE scanning needs it below
        // API 31. BLUETOOTH_SCAN is not declared with neverForLocation, so location stays
        // relevant on newer versions too.
        add(Manifest.permission.ACCESS_FINE_LOCATION)

        if (sdkInt >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_SCAN)
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
        }

        // NEARBY_WIFI_DEVICES arrived in API 33, not API 31. Requesting it on 31 or 32
        // silently yields a permanent denial, because the platform does not know it.
        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
    }

    /**
     * @param permission a permission name, normally one from [forSdk].
     * @return what it is and why the sample needs it, for the denial dialog.
     */
    fun describe(permission: String): String = when (permission) {
        Manifest.permission.CAMERA -> "Camera - required to scan QR codes and PDF417 barcodes"
        Manifest.permission.ACCESS_FINE_LOCATION -> "Location - required for Wi-Fi Aware and BLE scanning"
        Manifest.permission.BLUETOOTH_SCAN -> "Bluetooth scan - required to discover a holder device"
        Manifest.permission.BLUETOOTH_CONNECT -> "Bluetooth connect - required for BLE data transfer"
        Manifest.permission.BLUETOOTH_ADVERTISE -> "Bluetooth advertise - required for BLE peripheral mode"
        Manifest.permission.NEARBY_WIFI_DEVICES -> "Nearby Wi-Fi devices - required for Wi-Fi Aware transfer"
        else -> permission.substringAfterLast('.')
    }
}
